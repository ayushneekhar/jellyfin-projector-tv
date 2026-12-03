package com.neekhar.jellyfinprojectortv.ui.player

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.SyncPlayStatusBadge
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayPlayerCommand
import com.neekhar.jellyfinprojectortv.ui.syncplay.SyncPlaySidePanel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.abs

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    jellyfinApi: JellyfinApiClient,
    okHttpClient: OkHttpClient,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val syncPlayState by viewModel.syncPlayManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val latestState by rememberUpdatedState(state)
    val latestSyncPlay by rememberUpdatedState(syncPlayState)
    val latestOnExit by rememberUpdatedState(onExit)

    var interactionTick by remember { mutableIntStateOf(0) }
    var exoTracksVersion by remember { mutableIntStateOf(0) }
    var pendingSeekTargetMs by remember { mutableStateOf<Long?>(null) }
    var pendingSeekDeltaMs by remember { mutableLongStateOf(0L) }
    var seekCommitJob by remember { mutableStateOf<Job?>(null) }
    var scheduledUnpauseJob by remember { mutableStateOf<Job?>(null) }

    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }

    // Keep projector screen awake while playing
    DisposableEffect(Unit) {
        val act = context as? Activity
        act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Build ExoPlayer with Jellyfin FFmpeg extension decoder + OkHttpDataSource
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

        ExoPlayer.Builder(
            context,
            DefaultRenderersFactory(context)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                .setEnableDecoderFallback(true),
        )
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    // ExoPlayer Listener
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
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

    // Apply incoming SyncPlay commands deterministically to ExoPlayer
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
            }
        }
    }

    // Load MediaItem whenever streamUrl or streamVersion changes
    LaunchedEffect(state.streamUrl, state.streamVersion) {
        val uriStr = state.streamUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val subConfigs = state.subtitleTracks
            .filter { !state.isHls || it.isExternal || it.id == state.selectedSubtitleId }
            .map { sub ->
                var flags = 0
                if (sub.isDefault) flags = flags or C.SELECTION_FLAG_DEFAULT
                if (sub.isForced) flags = flags or C.SELECTION_FLAG_FORCED
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.deliveryUri))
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
        exoPlayer.playbackParameters = PlaybackParameters(
            if (syncPlayState.joined) syncPlayState.driftSpeed else 1.0f,
            1.0f,
        )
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

    // 500ms position & SyncPlay drift tick loop
    LaunchedEffect(exoPlayer, state.streamUrl) {
        if (state.streamUrl == null) return@LaunchedEffect
        while (true) {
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
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    // Focus play/pause when HUD opens; focus root when HUD hides
    LaunchedEffect(state.controlsVisible, state.activeDrawer) {
        if (state.activeDrawer == PlayerDrawer.NONE) {
            if (state.controlsVisible) {
                delay(60L)
                runCatching { playPauseFocusRequester.requestFocus() }
            } else {
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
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
            delay(420L)
            val target = pendingSeekTargetMs ?: return@launch
            pendingSeekTargetMs = null
            pendingSeekDeltaMs = 0L
            if (latestSyncPlay.joined) {
                viewModel.syncPlayManager.requestSeek(target)
            } else {
                exoPlayer.seekTo(target)
                viewModel.onUserSeek(target)
            }
        }
    }

    BackHandler {
        when {
            state.activeDrawer != PlayerDrawer.NONE -> viewModel.closeDrawer()
            state.controlsVisible && state.isPlaying -> {
                viewModel.setControlsVisible(false)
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
        // Video surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    setBackgroundColor(AndroidColor.BLACK)
                    subtitleView?.apply {
                        setStyle(
                            CaptionStyleCompat(
                                AndroidColor.WHITE,
                                AndroidColor.argb(170, 0, 0, 0),
                                AndroidColor.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                AndroidColor.BLACK,
                                null,
                            ),
                        )
                        setFractionalTextSize(0.056f)
                    }
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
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
                                    viewModel.loadItem(id, overrideStartMs = state.currentPositionMs)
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

        // Seek delta indicator pill while stepping
        if (pendingSeekTargetMs != null && pendingSeekDeltaMs != 0L) {
            val deltaSec = pendingSeekDeltaMs / 1_000L
            val label = if (deltaSec > 0) "+${deltaSec}s" else "${deltaSec}s"
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(TvColors.hudPanel)
                    .border(1.dp, TvColors.accent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = label,
                        color = TvColors.accent,
                        style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = Formatters.formatDurationMs(pendingSeekTargetMs!!),
                        color = TvColors.text,
                        style = TabularNumStyle.copy(fontSize = 14.sp),
                    )
                }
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
                        ).joinToString(" · ")
                        Text(
                            text = specs,
                            color = TvColors.textDim,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                        )
                    }
                    syncPlayState.statusChip?.let { chip ->
                        SyncPlayStatusBadge(chip = chip)
                    }
                }

                // Bottom HUD bar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(TvColors.hudPanel)
                        .padding(horizontal = 36.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Progress bar + timestamps
                    val displayPos = pendingSeekTargetMs ?: state.currentPositionMs
                    val dur = state.durationMs.coerceAtLeast(1L)
                    val progressFrac = (displayPos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    val bufferedFrac = (state.bufferedPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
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
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = Formatters.formatDurationMs(displayPos),
                                color = TvColors.text,
                                style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            )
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
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                                    label = "Next Ep",
                                    onClick = { viewModel.playNextEpisodeNow() },
                                    variant = TvButtonVariant.Secondary,
                                    icon = Icons.Rounded.SkipNext,
                                    compact = true,
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (state.audioTracks.size > 1) {
                                TvButton(
                                    label = "Audio",
                                    onClick = { viewModel.openDrawer(PlayerDrawer.AUDIO) },
                                    variant = TvButtonVariant.Secondary,
                                    icon = Icons.Rounded.Audiotrack,
                                    compact = true,
                                )
                            }
                            if (state.subtitleTracks.isNotEmpty()) {
                                TvButton(
                                    label = "Subtitles",
                                    onClick = { viewModel.openDrawer(PlayerDrawer.SUBTITLES) },
                                    variant = TvButtonVariant.Secondary,
                                    icon = Icons.Rounded.Subtitles,
                                    compact = true,
                                )
                            }
                            TvButton(
                                label = if (state.isHls) "Direct Play" else "HLS",
                                onClick = {
                                    if (state.isHls) viewModel.switchToDirectPlay() else viewModel.switchToHlsFallback()
                                },
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.Rounded.HighQuality,
                                compact = true,
                            )
                            TvButton(
                                label = if (syncPlayState.joined) "SyncPlay · On" else "SyncPlay",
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
                    .padding(end = 36.dp, bottom = if (state.controlsVisible) 140.dp else 36.dp)
                    .width(340.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(TvColors.surface)
                    .border(1.dp, TvColors.accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val countdown = state.nextEpisodeCountdownSec
                Text(
                    text = if (countdown != null) "UP NEXT IN ${countdown}s" else "UP NEXT",
                    color = TvColors.accent,
                    style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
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

        // Side Drawers (Audio, Subtitles, SyncPlay)
        when (state.activeDrawer) {
            PlayerDrawer.AUDIO -> {
                TrackSelectionDrawer(
                    title = "Audio Track",
                    options = state.audioTracks.map { tr ->
                        TrackDrawerOption(
                            id = tr.streamIndex.toString(),
                            label = tr.label,
                            selected = tr.streamIndex == state.selectedAudioIndex,
                        )
                    },
                    onSelect = { opt ->
                        opt.id.toIntOrNull()?.let { viewModel.selectAudioTrack(it) }
                    },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.SUBTITLES -> {
                val options = buildList {
                    add(
                        TrackDrawerOption(
                            id = "__off__",
                            label = "Off",
                            selected = state.selectedSubtitleId == null,
                        ),
                    )
                    state.subtitleTracks.forEach { sub ->
                        add(
                            TrackDrawerOption(
                                id = sub.id,
                                label = sub.label,
                                selected = sub.id == state.selectedSubtitleId,
                            ),
                        )
                    }
                }
                TrackSelectionDrawer(
                    title = "Subtitles",
                    options = options,
                    onSelect = { opt ->
                        viewModel.selectSubtitleTrack(if (opt.id == "__off__") null else opt.id)
                    },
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

private data class TrackDrawerOption(
    val id: String,
    val label: String,
    val selected: Boolean,
)

@Composable
private fun TrackSelectionDrawer(
    title: String,
    options: List<TrackDrawerOption>,
    onSelect: (TrackDrawerOption) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.overlay),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(380.dp)
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    color = TvColors.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TvButton(
                    label = "Close",
                    onClick = onClose,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Close,
                    compact = true,
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(options, key = { it.id }) { opt ->
                    val shape = RoundedCornerShape(10.dp)
                    val isFirst = opt == options.firstOrNull()
                    Surface(
                        onClick = { onSelect(opt) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isFirst) Modifier.focusRequester(firstFocus) else Modifier),
                        shape = ClickableSurfaceDefaults.shape(shape = shape),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (opt.selected) TvColors.accentSoft else TvColors.surfaceRaised,
                            focusedContainerColor = TvColors.surfaceFocused,
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = Border(
                                BorderStroke(
                                    1.dp,
                                    if (opt.selected) TvColors.accent.copy(alpha = 0.6f) else TvColors.hairline,
                                ),
                                shape = shape,
                            ),
                            focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = shape),
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = opt.label,
                                color = if (opt.selected) TvColors.accent else TvColors.text,
                                fontSize = 14.sp,
                                fontWeight = if (opt.selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (opt.selected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = TvColors.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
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

    val matchedGroup = textGroups.firstOrNull { group ->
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
