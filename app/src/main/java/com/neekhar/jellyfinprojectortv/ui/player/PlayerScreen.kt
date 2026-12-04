package com.neekhar.jellyfinprojectortv.ui.player

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.neekhar.jellyfinprojectortv.core.storage.AudioBoostMode
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleBgStyle
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.IdleStage
import com.neekhar.jellyfinprojectortv.core.ui.IdleTracker
import com.neekhar.jellyfinprojectortv.core.ui.SyncPlayStatusBadge
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.TrickplayInfo
import com.neekhar.jellyfinprojectortv.data.syncplay.RemotePlaystateAction
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayPlayerCommand
import com.neekhar.jellyfinprojectortv.ui.syncplay.SyncPlaySidePanel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    jellyfinApi: JellyfinApiClient,
    okHttpClient: OkHttpClient,
    idleTracker: IdleTracker,
    idleStage: IdleStage,
    onExit: () -> Unit,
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

    var interactionTick by remember { mutableIntStateOf(0) }
    var exoTracksVersion by remember { mutableIntStateOf(0) }
    var audioSessionId by remember { mutableIntStateOf(C.AUDIO_SESSION_ID_UNSET) }
    var pendingSeekTargetMs by remember { mutableStateOf<Long?>(null) }
    var pendingSeekDeltaMs by remember { mutableLongStateOf(0L) }
    var seekCommitJob by remember { mutableStateOf<Job?>(null) }
    var scheduledUnpauseJob by remember { mutableStateOf<Job?>(null) }

    val audioDelayMsRef = remember { AtomicLong(0L) }
    LaunchedEffect(state.playerPrefs.audioDelayMs) {
        audioDelayMsRef.set(state.playerPrefs.audioDelayMs)
    }

    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val skipPillFocusRequester = remember { FocusRequester() }

    val trickplayTileCache = remember(okHttpClient, jellyfinApi) {
        TrickplayTileCache(
            httpClient = okHttpClient,
            authHeaderProvider = { jellyfinApi.buildAuthHeader() },
        )
    }
    LaunchedEffect(state.item?.id, state.item?.mediaSourceId) {
        trickplayTileCache.clear()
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

    // Build ExoPlayer with Jellyfin FFmpeg decoder + ForwardingAudioSink for ±500ms BT lip-sync delay
    val exoPlayer = remember(context, okHttpClient) {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setDefaultRequestProperties(
                mapOf("Authorization" to jellyfinApi.buildAuthHeader()),
            )
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 2_000,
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
                        if (posUs == AudioSink.CURRENT_POSITION_NOT_SET) return posUs
                        val offsetUs = audioDelayMsRef.get() * 1_000L
                        return (posUs + offsetUs).coerceAtLeast(0L)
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
                viewModel.onPlayerError(error.message ?: error.errorCodeName)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            scheduledUnpauseJob?.cancel()
            seekCommitJob?.cancel()
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            viewModel.reportStopSync(explicitPositionMs = pos.takeIf { it > 0L })
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Pause on background
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                exoPlayer.pause()
                viewModel.reportStopSync(explicitPositionMs = pos.takeIf { it > 0L })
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

    val stepSeekBy: (Long) -> Unit = { deltaMs ->
        val dur = latestState.durationMs
        val base = pendingSeekTargetMs ?: exoPlayer.currentPosition.coerceAtLeast(0L)
        val next = (base + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        pendingSeekTargetMs = next
        pendingSeekDeltaMs += deltaMs
        viewModel.setControlsVisible(true)
        interactionTick++

        seekCommitJob?.cancel()
        seekCommitJob = scope.launch {
            delay(460L)
            val target = pendingSeekTargetMs ?: return@launch
            pendingSeekTargetMs = null
            pendingSeekDeltaMs = 0L
            seekToPosition(target)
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
                            exoPlayer.pause()
                            viewModel.reportStopSync(exoPlayer.currentPosition.coerceAtLeast(0L))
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

    // Load MediaItem whenever streamUrl or streamVersion changes
    LaunchedEffect(state.streamUrl, state.streamVersion) {
        val uriStr = state.streamUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        // Only attach VTT sidecars for text subtitles; embedded bitmap tracks (PGS/VobSub) decode natively in Direct Play!
        val subConfigs = state.subtitleTracks
            .filter { it.isTextSubtitle && it.deliveryUri.isNotBlank() }
            .filter { !state.isHls || it.isExternal || it.id == state.selectedSubtitleId }
            .map { sub ->
                val effectiveUri = if (state.shiftedSubtitleTrackId == sub.id && !state.shiftedSubtitleUri.isNullOrBlank()) {
                    state.shiftedSubtitleUri!!
                } else {
                    sub.deliveryUri
                }
                var flags = 0
                if (sub.isDefault) flags = flags or C.SELECTION_FLAG_DEFAULT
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
        exoPlayer.setMediaItem(builder.build(), state.startPositionMs.coerceAtLeast(0L))
        val targetSpeed = if (syncPlayState.joined) syncPlayState.driftSpeed else state.playbackRate
        exoPlayer.playbackParameters = PlaybackParameters(targetSpeed, 1.0f)
        exoPlayer.playWhenReady = state.autoPlayOnLoad
        exoPlayer.prepare()
    }

    // Apply subtitle selection to ExoPlayer
    LaunchedEffect(state.selectedSubtitleId, state.subtitleTracks, exoTracksVersion) {
        applySubtitleSelection(
            player = exoPlayer,
            selectedSubtitleId = state.selectedSubtitleId,
            subtitleTracks = state.subtitleTracks,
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
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val pct = ((curVol * 100f) / maxVol.toFloat()).roundToInt().coerceIn(0, 100)
                val muted = am.isStreamMute(AudioManager.STREAM_MUSIC) || curVol == 0
                viewModel.updateDeviceAudioState(volumeLevel = pct, isMuted = muted)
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

    // Auto-hide HUD after 4.5s while playing and no drawer open
    LaunchedEffect(state.controlsVisible, state.isPlaying, state.activeDrawer, pendingSeekTargetMs, interactionTick) {
        if (state.controlsVisible &&
            state.isPlaying &&
            state.activeDrawer == PlayerDrawer.NONE &&
            pendingSeekTargetMs == null
        ) {
            delay(4_500L)
            viewModel.setControlsVisible(false)
            if (latestState.activeSegment != null) {
                runCatching { skipPillFocusRequester.requestFocus() }
            } else {
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
    }

    // Focus management when HUD opens/closes or Skip Intro pill appears
    LaunchedEffect(state.controlsVisible, state.activeDrawer, state.activeSegment?.startMs) {
        if (state.activeDrawer == PlayerDrawer.NONE) {
            if (state.controlsVisible) {
                delay(60L)
                runCatching { playPauseFocusRequester.requestFocus() }
            } else if (state.activeSegment != null) {
                delay(60L)
                runCatching { skipPillFocusRequester.requestFocus() }
            } else {
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
    }

    val skipActiveSegment: () -> Unit = {
        val seg = latestState.activeSegment
        if (seg != null) {
            viewModel.dismissSegment(seg.startMs)
            seekToPosition(seg.endMs)
            viewModel.showToast("Skipped ${seg.type.shortName}")
        }
    }

    BackHandler {
        when {
            state.activeDrawer != PlayerDrawer.NONE -> viewModel.closeDrawer()
            state.controlsVisible && state.isPlaying -> {
                viewModel.setControlsVisible(false)
                runCatching { rootFocusRequester.requestFocus() }
            }
            !state.controlsVisible && state.activeSegment != null -> {
                viewModel.dismissSegment(state.activeSegment!!.startMs)
                runCatching { rootFocusRequester.requestFocus() }
            }
            else -> {
                scheduledUnpauseJob?.cancel()
                exoPlayer.pause()
                viewModel.reportStopSync(exoPlayer.currentPosition.coerceAtLeast(0L))
                latestOnExit()
            }
        }
    }

    var progressBarWidthPx by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.bg)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = keyEvent.nativeKeyEvent.keyCode

                // Global media remote keys work regardless of HUD state
                when (code) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    AndroidKeyEvent.KEYCODE_SPACE,
                    -> {
                        viewModel.setControlsVisible(true)
                        togglePlayPause()
                        return@onPreviewKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                        viewModel.setControlsVisible(true)
                        if (latestSyncPlay.joined) viewModel.syncPlayManager.requestUnpause() else exoPlayer.play()
                        interactionTick++
                        return@onPreviewKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        viewModel.setControlsVisible(true)
                        if (latestSyncPlay.joined) viewModel.syncPlayManager.requestPause() else exoPlayer.pause()
                        interactionTick++
                        return@onPreviewKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        stepSeekBy(-10_000L)
                        return@onPreviewKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        stepSeekBy(30_000L)
                        return@onPreviewKeyEvent true
                    }
                }

                // When drawer is open, let Compose focus navigate inside the drawer
                if (latestState.activeDrawer != PlayerDrawer.NONE) {
                    return@onPreviewKeyEvent false
                }

                // When HUD is hidden, intercept D-pad for instant remote control
                if (!latestState.controlsVisible) {
                    when (code) {
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                        AndroidKeyEvent.KEYCODE_ENTER,
                        -> {
                            if (latestState.activeSegment != null) {
                                skipActiveSegment()
                                return@onPreviewKeyEvent true
                            }
                            viewModel.setControlsVisible(true)
                            togglePlayPause()
                            return@onPreviewKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                            stepSeekBy(-10_000L)
                            return@onPreviewKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                            stepSeekBy(10_000L)
                            return@onPreviewKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_UP,
                        AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                        AndroidKeyEvent.KEYCODE_MENU,
                        -> {
                            viewModel.setControlsVisible(true)
                            interactionTick++
                            return@onPreviewKeyEvent true
                        }
                    }
                } else {
                    interactionTick++
                }
                false
            },
    ) {
        // Video surface with live AspectMode & SubtitleView styling
        val targetResizeMode = aspectModeToResizeMode(state.aspectMode)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = targetResizeMode
                    keepScreenOn = idleStage != IdleStage.AUTO_SLEEP
                    setBackgroundColor(AndroidColor.BLACK)
                    subtitleView?.let { applySubtitleViewPrefs(it, state.playerPrefs) }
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
                view.subtitleView?.let { applySubtitleViewPrefs(it, state.playerPrefs) }
            },
            modifier = Modifier.fillMaxSize(),
        )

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

        // Error overlay
        if (!state.error.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvColors.scrim),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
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
                            )
                        }
                        TvButton(
                            label = "Retry",
                            onClick = {
                                state.item?.id?.let { id ->
                                    viewModel.loadItem(
                                        itemId = id,
                                        overrideStartMs = state.currentPositionMs,
                                        preferredMediaSourceId = state.item?.mediaSourceId,
                                    )
                                }
                            },
                            variant = TvButtonVariant.Secondary,
                            icon = Icons.Rounded.Refresh,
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

        // Always-visible subtle SyncPlay badge in top-right even when HUD is hidden
        if (!state.controlsVisible && syncPlayState.joined) {
            syncPlayState.statusChip?.let { chip ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(24.dp),
                ) {
                    SyncPlayStatusBadge(chip = chip)
                }
            }
        }

        // Skip Intro / Recap / Credits floating pill (visible even when HUD is hidden)
        val activeSeg = state.activeSegment
        AnimatedVisibility(
            visible = activeSeg != null &&
                state.activeDrawer == PlayerDrawer.NONE &&
                state.error == null &&
                !state.showNextEpisodeCard,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = if (state.controlsVisible) 152.dp else 40.dp),
        ) {
            if (activeSeg != null) {
                TvButton(
                    label = activeSeg.type.skipLabel,
                    onClick = skipActiveSegment,
                    variant = TvButtonVariant.Primary,
                    icon = Icons.Rounded.FastForward,
                    modifier = Modifier.focusRequester(skipPillFocusRequester),
                )
            }
        }

        // Toast pill
        if (!state.toastMessage.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(TvColors.hudPanel)
                    .border(1.dp, TvColors.hairline, RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    text = state.toastMessage!!,
                    color = TvColors.text,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Main TV Player HUD
        AnimatedVisibility(
            visible = state.controlsVisible && state.activeDrawer == PlayerDrawer.NONE && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top HUD bar (solid dark panel, zero gradient)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(TvColors.hudPanel)
                        .padding(horizontal = 36.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TvButton(
                        label = "Back",
                        onClick = {
                            scheduledUnpauseJob?.cancel()
                            exoPlayer.pause()
                            viewModel.reportStopSync(exoPlayer.currentPosition.coerceAtLeast(0L))
                            onExit()
                        },
                        variant = TvButtonVariant.Ghost,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        compact = true,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.item?.displayTitle.orEmpty(),
                            color = TvColors.text,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val modeTag = if (state.isHls) "HLS Transcode" else "Direct Play"
                        val specs = listOfNotNull(
                            modeTag,
                            Formatters.formatResolution(state.item?.width, state.item?.height).takeIf { it.isNotEmpty() },
                            state.item?.videoCodec?.uppercase()?.takeIf { it.isNotBlank() },
                            state.item?.audioCodec?.uppercase()?.takeIf { it.isNotBlank() },
                            if (state.playerPrefs.audioBoostMode != AudioBoostMode.OFF) {
                                state.playerPrefs.audioBoostMode.label
                            } else {
                                null
                            },
                            if (state.playerPrefs.audioDelayMs != 0L) {
                                val sign = if (state.playerPrefs.audioDelayMs > 0) "+" else ""
                                "Audio ${sign}${state.playerPrefs.audioDelayMs}ms"
                            } else {
                                null
                            },
                            if (!syncPlayState.joined && abs(state.playbackRate - 1.0f) >= 0.02f) {
                                "${state.playbackRate}x"
                            } else {
                                null
                            },
                        ).joinToString(" · ")
                        Text(
                            text = specs,
                            color = TvColors.textDim,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    syncPlayState.statusChip?.let { chip ->
                        SyncPlayStatusBadge(chip = chip)
                    }
                }

                // Live Trickplay Scrub Preview Popup above the bottom HUD bar while seeking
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
                            .padding(start = 36.dp, bottom = 148.dp),
                    )
                }

                // Bottom HUD bar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(TvColors.hudPanel)
                        .padding(horizontal = 36.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Progress bar + chapter markers + timestamps
                    val displayPos = pendingSeekTargetMs ?: state.currentPositionMs
                    val dur = state.durationMs.coerceAtLeast(1L)
                    val progressFrac = (displayPos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    val bufferedFrac = (state.bufferedPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    val currentChapterName = remember(state.chapters, displayPos) {
                        state.chapterTitleAt(displayPos)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .onSizeChanged { progressBarWidthPx = it.width }
                                .clip(RoundedCornerShape(999.dp))
                                .background(TvColors.meterTrack),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(bufferedFrac)
                                    .fillMaxHeight()
                                    .background(TvColors.textFaint.copy(alpha = 0.55f)),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressFrac)
                                    .fillMaxHeight()
                                    .background(TvColors.accent),
                            )
                            // Chapter marker ticks
                            if (state.chapters.size > 1 && state.durationMs > 0L) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    state.chapters.forEach { ch ->
                                        if (ch.startMs > 0L && ch.startMs < state.durationMs) {
                                            val x = (ch.startMs.toFloat() / state.durationMs.toFloat()) * size.width
                                            drawRect(
                                                color = Color(0xCC000000),
                                                topLeft = androidx.compose.ui.geometry.Offset(x - 1f, 0f),
                                                size = androidx.compose.ui.geometry.Size(2.5f, size.height),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = Formatters.formatDurationMs(displayPos),
                                    color = TvColors.text,
                                    style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                )
                                if (!currentChapterName.isNullOrBlank()) {
                                    Text(
                                        text = currentChapterName,
                                        color = TvColors.textDim,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                text = Formatters.formatDurationMs(state.durationMs),
                                color = TvColors.textDim,
                                style = TabularNumStyle.copy(fontSize = 13.sp),
                            )
                        }
                    }

                    // Controls row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TvButton(
                                label = "-10s",
                                onClick = { stepSeekBy(-10_000L) },
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.Rounded.Replay10,
                                compact = true,
                            )
                            TvButton(
                                label = if (state.isPlaying) "Pause" else "Play",
                                onClick = togglePlayPause,
                                variant = TvButtonVariant.Primary,
                                icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                compact = true,
                                modifier = Modifier.focusRequester(playPauseFocusRequester),
                            )
                            TvButton(
                                label = "+10s",
                                onClick = { stepSeekBy(10_000L) },
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.Rounded.Forward10,
                                compact = true,
                            )
                            if (state.nextEpisode != null) {
                                TvButton(
                                    label = "Next",
                                    onClick = { viewModel.playNextEpisodeNow() },
                                    variant = TvButtonVariant.Secondary,
                                    icon = Icons.Rounded.SkipNext,
                                    compact = true,
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.chapters.isNotEmpty()) {
                                TvButton(
                                    label = "Chapters",
                                    onClick = { viewModel.openDrawer(PlayerDrawer.CHAPTERS) },
                                    variant = TvButtonVariant.Secondary,
                                    icon = Icons.Rounded.List,
                                    compact = true,
                                )
                            }
                            TvButton(
                                label = "Audio",
                                onClick = { viewModel.openDrawer(PlayerDrawer.AUDIO) },
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.Rounded.Audiotrack,
                                compact = true,
                            )
                            TvButton(
                                label = "Subs",
                                onClick = { viewModel.openDrawer(PlayerDrawer.SUBTITLES) },
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.Rounded.Subtitles,
                                compact = true,
                            )
                            TvButton(
                                label = state.aspectMode.label,
                                onClick = { viewModel.cycleAspectMode() },
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.Rounded.AspectRatio,
                                compact = true,
                            )
                            if ((state.item?.mediaSources?.size ?: 0) > 1) {
                                TvButton(
                                    label = "Version",
                                    onClick = { viewModel.openDrawer(PlayerDrawer.VERSIONS) },
                                    variant = TvButtonVariant.Secondary,
                                    icon = Icons.Rounded.Tune,
                                    compact = true,
                                )
                            }
                            TvButton(
                                label = if (state.isHls) "Direct" else "HLS",
                                onClick = {
                                    if (state.isHls) viewModel.switchToDirectPlay() else viewModel.switchToHlsFallback()
                                },
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.Rounded.HighQuality,
                                compact = true,
                            )
                            TvButton(
                                label = if (syncPlayState.joined) "Sync · On" else "SyncPlay",
                                onClick = { viewModel.openDrawer(PlayerDrawer.SYNCPLAY) },
                                variant = if (syncPlayState.joined) TvButtonVariant.Primary else TvButtonVariant.Secondary,
                                icon = Icons.Rounded.Group,
                                compact = true,
                            )
                        }
                    }
                }
            }
        }

        // Next Episode Up Next overlay
        if (state.showNextEpisodeCard && state.activeDrawer == PlayerDrawer.NONE) {
            val nextEp = state.nextEpisode!!
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = if (state.controlsVisible) 152.dp else 36.dp)
                    .width(340.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(TvColors.surface)
                    .border(1.dp, TvColors.accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val countdown = state.nextEpisodeCountdownSec
                Text(
                    text = if (countdown != null) "Up Next in ${countdown}s" else "Up Next",
                    color = TvColors.accent,
                    style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = nextEp.displayTitle,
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
                        modifier = Modifier.weight(1f),
                    )
                    TvButton(
                        label = "Cancel",
                        onClick = { viewModel.dismissNextEpisode() },
                        variant = TvButtonVariant.Secondary,
                        compact = true,
                    )
                }
            }
        }

        // Side Drawers
        when (state.activeDrawer) {
            PlayerDrawer.AUDIO -> {
                AudioSettingsDrawer(
                    audioTracks = state.audioTracks,
                    selectedAudioIndex = state.selectedAudioIndex,
                    prefs = state.playerPrefs,
                    playbackRate = state.playbackRate,
                    syncPlayJoined = syncPlayState.joined,
                    onSelectTrack = { viewModel.selectAudioTrack(it) },
                    onSelectBoost = { viewModel.setAudioBoostMode(it) },
                    onAdjustDelay = { viewModel.adjustAudioDelay(it) },
                    onResetDelay = { viewModel.resetAudioDelay() },
                    onSelectSpeed = { viewModel.setPlaybackRate(it) },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.SUBTITLES -> {
                SubtitlesSettingsDrawer(
                    subtitleTracks = state.subtitleTracks,
                    selectedSubtitleId = state.selectedSubtitleId,
                    subtitleOffsetMs = state.subtitleOffsetMs,
                    applyingOffset = state.applyingSubtitleOffset,
                    prefs = state.playerPrefs,
                    onSelectTrack = { viewModel.selectSubtitleTrack(it) },
                    onAdjustOffset = { viewModel.adjustSubtitleOffset(it) },
                    onResetOffset = { viewModel.resetSubtitleOffset() },
                    onSelectSize = { viewModel.setSubtitleSizeScale(it) },
                    onSelectBgStyle = { viewModel.setSubtitleBgStyle(it) },
                    onSelectMarginPct = { viewModel.setSubtitleBottomMarginPct(it) },
                    onOpenRemoteSearch = { viewModel.openRemoteSubtitleSearch() },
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
                    onBackToSubtitles = { viewModel.openDrawer(PlayerDrawer.SUBTITLES) },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.CHAPTERS -> {
                ChaptersDrawer(
                    chapters = state.chapters,
                    activeChapterIndex = state.activeChapterIndex,
                    onJumpToChapter = { ch ->
                        viewModel.closeDrawer()
                        seekToPosition(ch.startMs)
                    },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.VERSIONS -> {
                val sources = state.item?.mediaSources.orEmpty()
                VersionsDrawer(
                    sources = sources,
                    selectedSourceId = state.item?.mediaSourceId.orEmpty(),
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
    val thumbWidthDp = 200.dp
    val thumbHeightDp = if (trickplay != null && trickplay.width > 0 && trickplay.height > 0) {
        (200f * (trickplay.height.toFloat() / trickplay.width.toFloat())).coerceIn(92f, 136f).dp
    } else {
        112.dp
    }

    var popupWidthPx by remember { mutableIntStateOf(0) }
    val fallbackWidthPx = with(density) { (if (hasThumb) 212.dp else 132.dp).toPx() }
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

    Column(
        modifier = modifier
            .offset { IntOffset(clampedX.roundToInt(), 0) }
            .onSizeChanged { popupWidthPx = it.width }
            .widthIn(max = if (hasThumb) 216.dp else 200.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.surface)
            .border(1.dp, TvColors.accent.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .padding(if (hasThumb) 6.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (hasThumb && trickplay != null && frame != null) {
            Box(
                modifier = Modifier
                    .width(thumbWidthDp)
                    .height(thumbHeightDp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TvColors.bg),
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
                        color = TvColors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (deltaLabel.isNotEmpty()) {
                Text(
                    text = deltaLabel,
                    color = TvColors.accent,
                    style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            Text(
                text = Formatters.formatDurationMs(positionMs),
                color = TvColors.text,
                style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            )
        }

        if (!chapterTitle.isNullOrBlank()) {
            Text(
                text = chapterTitle,
                color = TvColors.textDim,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = thumbWidthDp),
            )
        }
    }
}

@OptIn(UnstableApi::class)
private fun aspectModeToResizeMode(mode: AspectMode): Int = when (mode) {
    AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
}

@OptIn(UnstableApi::class)
private fun applySubtitleViewPrefs(
    subtitleView: SubtitleView,
    prefs: PlayerPreferences,
) {
    val (bgColor, edgeType) = when (prefs.subtitleBgStyle) {
        SubtitleBgStyle.SEMI -> AndroidColor.argb(170, 0, 0, 0) to CaptionStyleCompat.EDGE_TYPE_OUTLINE
        SubtitleBgStyle.SOLID -> AndroidColor.argb(240, 0, 0, 0) to CaptionStyleCompat.EDGE_TYPE_NONE
        SubtitleBgStyle.OUTLINE -> AndroidColor.TRANSPARENT to CaptionStyleCompat.EDGE_TYPE_OUTLINE
        SubtitleBgStyle.NONE -> AndroidColor.TRANSPARENT to CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
    }
    subtitleView.setStyle(
        CaptionStyleCompat(
            AndroidColor.WHITE,
            bgColor,
            AndroidColor.TRANSPARENT,
            edgeType,
            AndroidColor.BLACK,
            null,
        ),
    )
    subtitleView.setFractionalTextSize(0.054f * prefs.subtitleSizeScale)
    subtitleView.setBottomPaddingFraction(prefs.subtitleBottomMarginPct / 100f)
}

@OptIn(UnstableApi::class)
private fun applySubtitleSelection(
    player: ExoPlayer,
    selectedSubtitleId: String?,
    subtitleTracks: List<PlayerSubtitleTrack>,
) {
    val builder = player.trackSelectionParameters.buildUpon()
    builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
    if (selectedSubtitleId == null) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        player.trackSelectionParameters = builder.build()
        return
    }

    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
    val textGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val targetSub = subtitleTracks.firstOrNull { it.id == selectedSubtitleId }

    val matchedGroup = if (targetSub?.isBitmapSubtitle == true) {
        // Embedded bitmap subtitle (PGS / VobSub / DVB) — match container text tracks directly
        val embeddedGroups = textGroups.filter { g ->
            (0 until g.length).none { idx -> g.getTrackFormat(idx).id?.startsWith("sub:") == true }
        }
        val bitmapGroups = embeddedGroups.filter { g ->
            (0 until g.length).any { idx ->
                val mime = g.getTrackFormat(idx).sampleMimeType.orEmpty()
                mime == MimeTypes.APPLICATION_PGS ||
                    mime == MimeTypes.APPLICATION_VOBSUB ||
                    mime == MimeTypes.APPLICATION_DVBSUBS
            }
        }.ifEmpty { embeddedGroups }

        val bitmapOrdinal = subtitleTracks
            .filter { it.isBitmapSubtitle }
            .indexOfFirst { it.id == selectedSubtitleId }

        bitmapGroups.firstOrNull { g ->
            targetSub.language.isNotBlank() && (0 until g.length).any { idx ->
                val lang = g.getTrackFormat(idx).language.orEmpty()
                lang.equals(targetSub.language, ignoreCase = true) ||
                    lang.take(2).equals(targetSub.language.take(2), ignoreCase = true)
            }
        } ?: bitmapGroups.getOrNull(bitmapOrdinal)
            ?: embeddedGroups.firstOrNull()
    } else {
        textGroups.firstOrNull { group ->
            (0 until group.length).any { idx ->
                val fmt = group.getTrackFormat(idx)
                fmt.id == selectedSubtitleId ||
                    (targetSub != null && !fmt.label.isNullOrBlank() && fmt.label == targetSub.label)
            }
        } ?: textGroups.firstOrNull { group ->
            targetSub != null && targetSub.language.isNotBlank() && (0 until group.length).any { idx ->
                val lang = group.getTrackFormat(idx).language.orEmpty()
                lang.equals(targetSub.language, ignoreCase = true) ||
                    lang.take(2).equals(targetSub.language.take(2), ignoreCase = true)
            }
        }
    }

    if (matchedGroup != null) {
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

    val matchedGroup = audioGroups.getOrNull(trackOrdinal)
        ?: audioGroups.firstOrNull { group ->
            targetEntry != null && targetEntry.language.isNotBlank() && (0 until group.length).any { idx ->
                val lang = group.getTrackFormat(idx).language.orEmpty()
                lang.equals(targetEntry.language, ignoreCase = true) ||
                    lang.take(2).equals(targetEntry.language.take(2), ignoreCase = true)
            }
        }
        ?: return

    val builder = player.trackSelectionParameters.buildUpon()
    builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
    builder.setOverrideForType(TrackSelectionOverride(matchedGroup.mediaTrackGroup, listOf(0)))
    player.trackSelectionParameters = builder.build()
}
